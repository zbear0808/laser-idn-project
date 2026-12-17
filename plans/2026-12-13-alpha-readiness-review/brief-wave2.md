# Alpha build, wave 2: shared lane brief

The rules are those of `brief-wave1.md` in this folder: the owner's all-★ (2026-12-13) covers every question in these plans, including the safety yes. Commits that touch the safety stage carry `Safety-reviewed: owner all-★ on <plan> <question>, 2026-12-13`. Run focused tests only. Your as-built note goes in your plan's folder. Never merge, rebase or push.

Wave 1 is on master (`f770308f`): dark-means-dark P1–P3, diagnostics, machine-settings, release-build P1–P3 and alpha-safety-gaps P0–P5. Re-check your plan's citations against it.
- The paths moved to `common/app_dirs.clj`. `addons/current-platform` is now `app-dirs/platform`.
- BLACKOUT is now the vibe engine's: `:vibe/blackout-on` (`engine/blackout-on`), and the light comes back only after a 1 s hold (`engine/restore-hold-ms`).
- The streaming engine sends three dark frames before each close (C-13).

**Lessons from wave 1.** The integration fixed about ten tests the lanes never ran. Before you reply, grep `test/` for every function, event key and UI text you changed, and run each namespace that names one, UI namespaces included.

## Lanes (all branch from master `<BASE>`)

| Lane | Worktree (`../laser-idn-worktrees/…`) | Branch | Plan and phases | Owns |
|---|---|---|---|---|
| sbd | `safe-by-default-p1p5` | `safe-by-default/p1-p5` | `plans/2026-12-03-safe-by-default/@5ad5a88d` P1–P5 | what its plan names: projector handlers (Add Manual, import, Remove/Forget), the audience/graphics switch pairing, Undo/Redo questions, the session check, `vibes/library.clj` audience gate |
| guard | `alpha-safety-gaps-p6p7` | `alpha-safety-gaps/p6-p7` | `plans/2026-12-13-alpha-safety-gaps/@5ad5a88d` P6–P7 | the show clock's wake gap, the kill latch (NEW ns), `app/create-app`'s dispatch wrapper, the engines' latch read |
| light | `first-light-all` | `first-light/all` | `plans/2026-12-03-honest-status/`: the wording phase first-light Q1 ★ names (P3 the scan result in words, the plain-words part of P1, grey for off, P4's empty-pane text); then `plans/2026-12-03-dark-means-dark/@5ad5a88d` P4 (words); then `plans/2026-12-13-first-light/@5ad5a88d` FL1, FL2, FL3, FL0 | the rig strip and projector cards' status text, discovery, the Check address request, `rig_strip.clj`, README's hardware table and First light walkthrough |
| recovery | `show-recovery-p1p3` | `show-recovery/p1-p3` | `plans/2026-12-13-show-recovery/@5ad5a88d` P1–P3 | the Palette and Path parse, `write-project!`'s read-back check, the recovery writer (NEW), the restore dialog (NEW), `inline_edit.clj`'s commit on blur (Q3 ★: build tech-debt/12 P3) |
| release | `release-build-p4p5` | `release-build/p4-p5` | `plans/2026-12-13-release-build/@5ad5a88d` P4–P5 | `.github/workflows/release.yml`, `build.clj`, NEW `INSTALL.md` with Known issues, README's install section, root `linux-install.sh` |

## Where the lanes touch

- sbd and guard both touch safety. sbd owns what starts light (lasers, zones, audience). guard owns what stops it (wake, latch).
- light and sbd both edit projector cards. light owns the status text; sbd owns On/Off and the questions.
- light and release both edit README. light owns the hardware table and First light; release owns the install section and the INSTALL.md link.
- release's Known issues lists what's still open at the end. Write it from `00-overview.md` § Phases "Known issues" and the wave 1 notes. The integrator updates it at the last land.
